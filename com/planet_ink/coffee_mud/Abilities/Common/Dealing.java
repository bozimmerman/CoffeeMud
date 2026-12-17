package com.planet_ink.coffee_mud.Abilities.Common;

import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.XMLLibrary.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;
import java.io.IOException;
import java.util.*;

/*
	Copyright 2026-2026 Bo Zimmerman

	Licensed under the Apache License, Version 2.0 (the "License");
	you may not use this file except in compliance with the License.
	You may obtain a copy of the License at

		http://www.apache.org/licenses/LICENSE-2.0

	Unless required by applicable law or agreed to in writing, software
	distributed under the License is distributed on an "AS IS" BASIS,
	WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
	See the License for the specific language governing permissions and
	limitations under the License.
*/

/**
 * A dealer in a particular type of goods, driven by the dealing recipe file.
 */
public class Dealing extends Merchant implements RecipeDriven
{
	protected static final int RCP_XLEVEL = 2;
	protected static final int RCP_ZAPPERMASK = 3;

	protected String dealership = "";
	protected final List<String> activeDealerships = new ArrayList<String>();
	protected final Map<String,Integer> buyOffers = new LinkedHashMap<String,Integer>();
	protected final Map<String,Integer> buyOnlyOffers = new LinkedHashMap<String,Integer>();

	@Override
	public String ID()
	{
		return "Dealing";
	}

	private final static String localizedName = CMLib.lang().L("Dealing");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[] triggerStrings = I(new String[] { "DEAL" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Shop and dealing XML/colh=XML).. ])";
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ECONOMIC;
	}

	@Override
	public List<List<String>> fetchRecipes()
	{
		return loadRecipes(getRecipeFilename());
	}

	@Override
	public String getRecipeFormat()
	{
		return "ITEM_NAME\tITEM_LEVEL\tXLEVEL\tZAPPERMASK";
	}

	@Override
	public String getRecipeFilename()
	{
		return "dealing.txt";
	}

	@Override
	public List<String> matchingRecipeNames(final String recipeName, final boolean beLoose)
	{
		final List<String> matches = new Vector<String>();
		for(final List<String> recipe : fetchRecipes())
		{
			if(recipe.size() <= RecipeDriven.RCP_FINALNAME)
				continue;
			final String name = recipe.get(RecipeDriven.RCP_FINALNAME).trim();
			if(name.equalsIgnoreCase(recipeName)
			||(beLoose && (name.toUpperCase().indexOf(recipeName.toUpperCase()) >= 0)))
			{
				if(!matches.contains(name))
					matches.add(name);
			}
		}
		return matches;
	}

	@Override
	public Pair<String,Integer> getDecodedItemNameAndLevel(final List<String> recipe)
	{
		final String name = (recipe.size() > RecipeDriven.RCP_FINALNAME) ? recipe.get(RecipeDriven.RCP_FINALNAME).trim() : "";
		final int level = (recipe.size() > RecipeDriven.RCP_LEVEL) ? CMath.s_int(recipe.get(RecipeDriven.RCP_LEVEL).trim()) : 0;
		return new Pair<String,Integer>(name, Integer.valueOf(level));
	}

	protected boolean recipeUnlocked(final MOB mob, final List<String> recipe)
	{
		if(recipe.size() <= RecipeDriven.RCP_LEVEL)
			return false;
		final int level = CMath.s_int(recipe.get(RecipeDriven.RCP_LEVEL).trim());
		if(mob.phyStats().level() < level)
			return false;
		if(recipe.size() > RCP_XLEVEL)
		{
			String xlevelStr = recipe.get(RCP_XLEVEL).trim();
			if(xlevelStr.startsWith("x") || xlevelStr.startsWith("X"))
				xlevelStr = xlevelStr.substring(1).trim();
			final int xlevel = CMath.s_int(xlevelStr);
			if((xlevel > 0) && (getX1Level(mob) < xlevel))
				return false;
		}
		return true;
	}

	protected String dealershipName(final String name, final MOB mob)
	{
		if((name == null)||(name.trim().length() == 0))
			return null;
		String exact = null;
		String loose = null;
		final String search = name.trim();
		for(final List<String> recipe : fetchRecipes())
		{
			if(recipe.size() <= RecipeDriven.RCP_FINALNAME)
				continue;
			final String recipeName = recipe.get(RecipeDriven.RCP_FINALNAME).trim();
			if(recipeName.length() == 0)
				continue;
			if(recipeName.equalsIgnoreCase(search))
			{
				exact = recipeName;
				break;
			}
			if((loose == null)&&(recipeName.toUpperCase().indexOf(search.toUpperCase()) >= 0))
				loose = recipeName;
		}
		final String chosen = (exact != null) ? exact : loose;
		if(chosen == null)
			return null;
		if(mob != null)
		{
			boolean anyUnlocked = false;
			for(final List<String> recipe : fetchRecipes())
			{
				if((recipe.size() > RecipeDriven.RCP_FINALNAME)
				&&recipe.get(RecipeDriven.RCP_FINALNAME).trim().equalsIgnoreCase(chosen)
				&&recipeUnlocked(mob,recipe))
				{
					anyUnlocked = true;
					break;
				}
			}
			if(!anyUnlocked)
				return null;
		}
		return chosen;
	}

	public List<String> activeDealerships()
	{
		return new ArrayList<String>(activeDealerships);
	}

	public boolean hasActiveDealership(final String name)
	{
		if(name == null)
			return false;
		for(final String d : activeDealerships)
		{
			if(d.equalsIgnoreCase(name))
				return true;
		}
		return false;
	}

	protected void addActiveDealership(final String name)
	{
		if((name == null)||(name.trim().length() == 0)||hasActiveDealership(name))
			return;
		activeDealerships.add(name.trim());
	}

	protected void removeActiveDealership(final String name)
	{
		if(name == null)
			return;
		for(final Iterator<String> d = activeDealerships.iterator(); d.hasNext();)
		{
			if(d.next().equalsIgnoreCase(name))
				d.remove();
		}
	}

	public boolean addDealershipType(final MOB mob, final String name)
	{
		final String chosen = dealershipName(name,mob);
		if(chosen == null)
			return false;
		addActiveDealership(chosen);
		return true;
	}

	public boolean removeDealershipType(final MOB mob, final String name)
	{
		final String chosen = dealershipName(name,null);
		if(chosen == null)
			return false;
		removeActiveDealership(chosen);
		return true;
	}

	protected boolean matchesDealership(final MOB mob, final Environmental E)
	{
		if((mob == null)||(E == null)||(activeDealerships.size() == 0))
			return false;
		for(final List<String> recipe : fetchRecipes())
		{
			if(recipe.size() <= RCP_ZAPPERMASK)
				continue;
			if(!hasActiveDealership(recipe.get(RecipeDriven.RCP_FINALNAME).trim()))
				continue;
			if(!recipeUnlocked(mob,recipe))
				continue;
			final String mask = recipe.get(RCP_ZAPPERMASK).trim();
			if((mask.length() == 0)||CMLib.masking().maskCheck(mask,E,true))
				return true;
		}
		return false;
	}

	protected boolean matchesOfferWord(final Environmental E, final String word)
	{
		if((affected instanceof MOB)&&(!word.equalsIgnoreCase("Dealer")))
		{
			for(final List<String> recipe : fetchRecipes())
			{
				if(recipe.size() <= RCP_ZAPPERMASK)
					continue;
				if(!recipeUnlocked((MOB)affected, recipe))
					continue;
				boolean nameMatch = false;
				for(final String nameWord : CMParms.parse(recipe.get(RecipeDriven.RCP_FINALNAME)))
				{
					if(nameWord.equalsIgnoreCase(word))
					{
						nameMatch = true;
						break;
					}
				}
				if((nameMatch)&&CMLib.masking().maskCheck(recipe.get(RCP_ZAPPERMASK).trim(),E,true))
					return true;
			}
		}
		final StringBuilder mask = new StringBuilder("");
		final String upper = word.toUpperCase();
		mask.append("-SUBNAMES +*").append(word).append("*");
		mask.append(" +OR -MATERIAL +").append(upper);
		mask.append(" +OR -CLASSTYPE +").append(CMStrings.capitalizeFirstLetter(word));
		for(final String desc : Weapon.CLASS_DESCS)
		{
			if(desc.equalsIgnoreCase(word))
			{
				mask.append(" +OR -CLASSTYPE +Weapon -WEAPONCLASS +").append(upper);
				break;
			}
		}
		for(final Enumeration<Race> r = CMClass.races(); r.hasMoreElements();)
		{
			final Race R = r.nextElement();
			if(R.racialCategory().equalsIgnoreCase(word))
			{
				mask.append(" +OR -CLASSTYPE +com.planet_ink.coffee_mud.MOBS.interfaces.MOB -PLAYER -RACECAT +").append(R.racialCategory().toUpperCase());
				break;
			}
		}
		return CMLib.masking().maskCheck(mask.toString(),E,true);
	}

	protected boolean matchesOffers(final Map<String,Integer> offers, final Environmental E)
	{
		if(E == null)
			return false;
		for(final String keyword : offers.keySet())
		{
			boolean allMatch = true;
			for(final String word : CMParms.parse(keyword))
			{
				if(word.length() == 0)
					continue;
				if(!matchesOfferWord(E,word))
				{
					allMatch = false;
					break;
				}
			}
			if(allMatch)
				return true;
		}
		return false;
	}

	@Override
	public boolean doISellThis(final Environmental thisThang)
	{
		if(!(affected instanceof MOB))
			return false;
		final MOB mob = (MOB)affected;
		return matchesDealership(mob,thisThang)
			|| matchesOffers(buyOffers,thisThang)
			|| matchesOffers(buyOnlyOffers,thisThang);
	}

	@Override
	protected boolean canSell(final MOB mob, final Environmental E)
	{
		if(E instanceof Item)
		{
			if(!CMLib.law().mayOwnThisItem(mob,E))
				return false;
		}
		else
		if((!(E instanceof MOB))||(((MOB)E).isPlayer()))
			return false;
		if(!matchesDealership(mob,E)
		&&(!matchesOffers(buyOffers,E))
		&&(!matchesOffers(buyOnlyOffers,E)))
			return false;
		return true;
	}

	@Override
	public String text()
	{
		final StringBuilder str = new StringBuilder(super.text());
		str.append("<DEALING>");
		str.append(CMLib.xml().convertXMLtoTag("DDEALERSHIP", dealership));
		for(final Map.Entry<String,Integer> e : buyOffers.entrySet())
		{
			str.append("<DBUY>");
			str.append(CMLib.xml().convertXMLtoTag("DKEY", e.getKey()));
			str.append(CMLib.xml().convertXMLtoTag("DPRICE", e.getValue().toString()));
			str.append("</DBUY>");
		}
		for(final Map.Entry<String,Integer> e : buyOnlyOffers.entrySet())
		{
			str.append("<DBUYONLY>");
			str.append(CMLib.xml().convertXMLtoTag("DKEY", e.getKey()));
			str.append(CMLib.xml().convertXMLtoTag("DPRICE", e.getValue().toString()));
			str.append("</DBUYONLY>");
		}
		str.append("</DEALING>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		super.setMiscText(text);
		dealership = "";
		activeDealerships.clear();
		buyOffers.clear();
		buyOnlyOffers.clear();
		if((text != null)&&(text.length() > 0))
		{
			final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text);
			if(xmlV != null)
			{
				final List<XMLTag> dealingV = CMLib.xml().getContentsFromPieces(xmlV, "DEALING");
				if(dealingV != null)
				{
					final String dealershipStr = CMLib.xml().getValFromPieces(dealingV, "DDEALERSHIP");
					if(dealershipStr != null)
					{
						dealership = dealershipStr.trim();
						if(dealership.length() > 0)
							addActiveDealership(dealership);
					}
					for(final XMLTag tag : dealingV)
					{
						if((tag == null)||(tag.contents() == null))
							continue;
						if(tag.tag().equalsIgnoreCase("DBUY")||tag.tag().equalsIgnoreCase("DBUYONLY"))
						{
							final String key = tag.getValFromPieces("DKEY");
							final String priceStr = tag.getValFromPieces("DPRICE");
							if((key == null)||(key.length() == 0))
								continue;
							final int price = (priceStr != null) ? CMath.s_int(priceStr) : 0;
							if(tag.tag().equalsIgnoreCase("DBUY"))
								buyOffers.put(key,Integer.valueOf(price));
							else
								buyOnlyOffers.put(key,Integer.valueOf(price));
						}
					}
				}
			}
		}
	}

	protected String priceString(final MOB mob, final int price)
	{
		if(price <= 0)
			return "*";
		return CMLib.beanCounter().abbreviatedPrice(mob,price);
	}

	protected String getDealList(final MOB mob)
	{
		final StringBuilder str = new StringBuilder("");
		if(activeDealerships.size() == 0)
			str.append(L("You are not currently dealing in anything.\n\r"));
		else
			str.append(L("You are currently dealing in @x1.\n\r",CMParms.combineWith(activeDealerships,',')));
		final List<Environmental> stock = new ArrayList<Environmental>();
		final Iterator<Environmental> i = getShop().getStoreInventory();
		while(i.hasNext())
			stock.add(i.next());
		if(stock.size() > 0)
			str.append(CMLib.coffeeShops().composeFormattedListInventory(mob,mob,stock,0,this,getShop(),""));
		for(final Map.Entry<String,Integer> e : buyOffers.entrySet())
			str.append(L("(@x1: @x2)\n\r",e.getKey(),priceString(mob,e.getValue().intValue())));
		for(final Map.Entry<String,Integer> e : buyOnlyOffers.entrySet())
			str.append(L("[@x1: @x2]\n\r",e.getKey(),priceString(mob,e.getValue().intValue())));
		return str.toString();
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		makeActive(mob);
		final Room R = mob.location();
		if(R == null)
			return false;
		final List<String> cmds = new ArrayList<String>(commands);
		if((cmds.size() == 0)||((cmds.size() == 1)&&(cmds.get(0).trim().length() == 0)))
		{
			if(activeDealerships.size() == 0)
			{
				final List<String> seen = new ArrayList<String>();
				for(final List<String> recipe : fetchRecipes())
				{
					if(recipe.size() <= RecipeDriven.RCP_FINALNAME)
						continue;
					final String name = recipe.get(RecipeDriven.RCP_FINALNAME).trim();
					if(name.length() == 0)
						continue;
					boolean already = false;
					for(final String s : seen)
					{
						if(s.equalsIgnoreCase(name))
							already = true;
					}
					if(already)
						continue;
					seen.add(name);
					if(dealershipName(name,mob) == null)
						continue;
					boolean take = false;
					if(mob.session() != null)
					{
						try
						{
							take = mob.session().confirm(L("Take up the @x1 dealership (y/N)? ",name),"y");
						}
						catch(final IOException e)
						{
							take = false;
						}
					}
					if(take)
					{
						if(dealership.length() > 0)
							removeActiveDealership(dealership);
						dealership = name;
						addActiveDealership(dealership);
						commonTelL(mob,"You are now dealing in @x1.",dealership);
						break;
					}
				}
			}
			if(activeDealerships.size() == 0)
			{
				final StringBuilder avail = new StringBuilder("");
				for(final List<String> recipe : fetchRecipes())
				{
					if(recipe.size() <= RecipeDriven.RCP_FINALNAME)
						continue;
					final String name = recipe.get(RecipeDriven.RCP_FINALNAME).trim();
					if((name.length() > 0)&&(avail.indexOf(name) < 0))
					{
						if(avail.length() > 0)
							avail.append(", ");
						avail.append(name);
					}
				}
				commonTelL(mob,"You are not currently dealing in anything. Available dealerships: @x1",avail.toString());
				return false;
			}
			mob.tell(getDealList(mob));
			return true;
		}
		final String cmd = cmds.get(0);
		if(cmd.equalsIgnoreCase("list"))
		{
			if(cmds.size() == 1)
			{
				mob.tell(getDealList(mob));
				return true;
			}
			final List<String> sub = new ArrayList<String>(cmds);
			sub.remove(0);
			if(activeDealerships.size() == 0)
			{
				commonFaiL(mob,commands,"You must first select a dealership.");
				return false;
			}
			if(sub.size() > 0)
			{
				boolean hasPrice = false;
				if(sub.size() > 1)
				{
					final String last = sub.get(sub.size()-1);
					if(CMath.isInteger(last)
					||(CMLib.english().parseNumPossibleGold(mob,last) > 0))
						hasPrice = true;
				}
				if(!hasPrice)
				{
					final String itemName = CMParms.combine(sub,0);
					Environmental E = mob.fetchItem(null,Wearable.FILTER_UNWORNONLY,itemName);
					if(E == null)
						E = R.fetchInhabitant(itemName);
					if(E == null)
						E = mob.findAbility(itemName);
					if((E != null)&&(getShop().numberInStock(mob,E)<=0))
					{
						int val = CMLib.coffeeShops().sellingPrice(mob,null,E,this,getShop(),false).priceI();
						if(val <= 0)
							val = 1;
						sub.add(Integer.toString(val));
					}
				}
			}
			return super.invoke(mob,sub,givenTarget,auto,asLevel);
		}
		if(cmd.equalsIgnoreCase("remove")||cmd.equalsIgnoreCase("delete"))
		{
			if(cmds.size() == 1)
			{
				commonFaiL(mob,commands,"Remove what item from the list?");
				return false;
			}
			final String itemName = CMParms.combine(cmds,1);
			boolean removedOffer = false;
			for(final Iterator<String> k = buyOffers.keySet().iterator(); k.hasNext();)
			{
				final String key = k.next();
				if(key.equalsIgnoreCase(itemName)||(key.toUpperCase().indexOf(itemName.toUpperCase()) >= 0))
				{
					k.remove();
					removedOffer = true;
				}
			}
			for(final Iterator<String> k = buyOnlyOffers.keySet().iterator(); k.hasNext();)
			{
				final String key = k.next();
				if(key.equalsIgnoreCase(itemName)||(key.toUpperCase().indexOf(itemName.toUpperCase()) >= 0))
				{
					k.remove();
					removedOffer = true;
				}
			}
			if(getShop().doIHaveThisInStock(itemName,mob))
				return super.invoke(mob,cmds,givenTarget,auto,asLevel);
			if(removedOffer)
			{
				commonTelL(mob,"'@x1' has been removed from your dealing list.",itemName);
				return true;
			}
			return super.invoke(mob,cmds,givenTarget,auto,asLevel);
		}
		if(cmd.equalsIgnoreCase("buy")||cmd.equalsIgnoreCase("buyonly"))
		{
			if(cmds.size() < 2)
			{
				commonFaiL(mob,commands,"@x1 what item?",cmd.toLowerCase());
				return false;
			}
			int price = 0;
			final List<String> parts = new ArrayList<String>(cmds.subList(1,cmds.size()));
			if(parts.size() > 1)
			{
				final String priceStr = parts.get(parts.size()-1);
				double val = -1;
				if(CMath.isInteger(priceStr))
					val = CMath.s_int(priceStr);
				else
				{
					final long numberCoins = CMLib.english().parseNumPossibleGold(mob,priceStr);
					if(numberCoins > 0)
					{
						final String currency = CMLib.english().parseNumPossibleGoldCurrency(mob,priceStr);
						final double denom = CMLib.english().parseNumPossibleGoldDenomination(mob,currency,priceStr);
						if(denom > 0.0)
							val = CMath.mul(numberCoins,denom);
					}
				}
				if(val > 0)
				{
					price = (int)Math.round(val);
					parts.remove(parts.size()-1);
				}
			}
			final String keyword = CMParms.combine(parts,0).trim();
			if(keyword.length() == 0)
			{
				commonFaiL(mob,commands,"@x1 what item?",cmd.toLowerCase());
				return false;
			}
			if(cmd.equalsIgnoreCase("buy"))
				buyOffers.put(keyword,Integer.valueOf(price));
			else
				buyOnlyOffers.put(keyword,Integer.valueOf(price));
			commonTelL(mob,"You are now willing to @x1 @x2 for @x3.",
				cmd.equalsIgnoreCase("buy")?"buy and sell":"buy only",keyword,priceString(mob,price));
			return true;
		}
		final String chosen = dealershipName(cmd,mob);
		if(chosen != null)
		{
			if(dealership.length() > 0)
				removeActiveDealership(dealership);
			dealership = chosen;
			addActiveDealership(dealership);
			commonTelL(mob,"You are now dealing in @x1.",dealership);
			mob.tell(getDealList(mob));
			return true;
		}
		commonFaiL(mob,commands,"'@x1' is not something you know how to deal in.",cmd);
		return false;
	}
}
