package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.interfaces.CostDef.CostType;
import com.planet_ink.coffee_mud.Libraries.interfaces.ShoppingLibrary.BuySellFlag;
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
 * Opens the monger's shop to wholesale sellers, even while the monger is away.
 * Sellers offer packaged lots, which the monger buys at a reduced price
 * following Wholesaling logic, keeping the goods unpackaged on the shop
 * shelves.  The monger may remove sold goods as packaged lots again.
 */
public class Wholebuying extends Merchant
{
	public Wholebuying()
	{
		super();
		super.whatIsSoldMask = ShopKeeper.DEAL_ANYTHING;
	}

	@Override
	public String ID()
	{
		return "Wholebuying";
	}

	private final static String	localizedName	= CMLib.lang().L("Wholebuying");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "WHOLEBUY", "WHOLEBUYING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public int usageType()
	{
		return Ability.USAGE_MANA;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	@Override
	protected int canAffectCode()
	{
		return Ability.CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_INFLUENTIAL;
	}

	private enum Action
	{
		OPEN,
		OFF,
		LIST,
		SETMIN,
		REMOVE
	}

	protected boolean	open		= false;
	protected int		minQuantity	= 20;

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Shop and wholebuying XML/colh=XML).. ])";
	}

	@Override
	public String text()
	{
		final StringBuilder str = new StringBuilder(super.text());
		str.append("<WHOLEBUY>");
		str.append(CMLib.xml().convertXMLtoTag("WOPEN", open));
		str.append(CMLib.xml().convertXMLtoTag("WMIN", minQuantity));
		str.append("</WHOLEBUY>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		super.setMiscText(text);
		boolean newOpen = open;
		int newMin = minQuantity;
		if((text != null)&&(text.length() > 0))
		{
			final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text);
			if(xmlV != null)
			{
				final List<XMLTag> wbV = CMLib.xml().getContentsFromPieces(xmlV, "WHOLEBUY");
				if(wbV != null)
				{
					final String openStr = CMLib.xml().getValFromPieces(wbV, "WOPEN");
					final String minStr = CMLib.xml().getValFromPieces(wbV, "WMIN");
					if(openStr != null)
						newOpen = CMath.s_bool(openStr);
					if((minStr != null)&&(CMath.s_int(minStr) > 0))
						newMin = CMath.s_int(minStr);
				}
			}
		}
		open = newOpen;
		minQuantity = newMin;
	}

	@Override
	protected boolean isActive(final MOB mob)
	{
		if(!open)
			return false;
		return super.isActive(mob);
	}

	@Override
	public boolean autoInvocation(final MOB mob, final boolean force)
	{
		final boolean res = super.autoInvocation(mob, force);
		if(res&&open)
		{
			final Ability eff = mob.fetchEffect(ID());
			if(eff instanceof Wholebuying)
			{
				((Wholebuying)eff).open = true;
				((Wholebuying)eff).minQuantity = minQuantity;
			}
			makeActive(mob);
		}
		return res;
	}

	protected int getLotCount(final Environmental tool)
	{
		if(tool instanceof PackagedItems)
			return ((PackagedItems)tool).numberOfItemsInPackage();
		if(tool instanceof AutoBundler)
			return ((AutoBundler)tool).getBundleSize();
		if(tool instanceof Item)
			return 1;
		return 0;
	}

	protected double getWholebuyPrice(final MOB merchantM, final MOB sellerM, final Environmental tool)
	{
		if(!(tool instanceof Item))
			return 0.0;
		final Item lotI = (Item)tool;
		final int count = getLotCount(lotI);
		if(count < 1)
			return 0.0;
		final Environmental lotPricingI;
		if((lotI instanceof AutoBundler)
		&&(!(lotI instanceof PackagedItems))
		&&(!(lotI instanceof RawMaterial)))
			lotPricingI = (Item)lotI.copyOf();
		else
			lotPricingI = lotI;
		final Cost lotCost = CMLib.coffeeShops().pawningPrice(merchantM, sellerM, lotPricingI, this);
		final double lotOfferD = ((lotCost != null)&&(lotCost.type() == CostType.GOLD)) ? lotCost.priceD() : 0.0;
		final Item unitPricingI;
		if(lotI instanceof PackagedItems)
		{
			unitPricingI = ((PackagedItems)lotI).peekFirstItem();
			if(unitPricingI == null)
				return 0.0;
		}
		else
		{
			unitPricingI = (Item)lotI.copyOf();
			if(unitPricingI instanceof RawMaterial)
			{
				unitPricingI.basePhyStats().setWeight(1);
				unitPricingI.phyStats().setWeight(1);
				final int bv = unitPricingI.baseGoldValue();
				if(bv > count)
					unitPricingI.setBaseValue((int)Math.round(bv / (double)count));
				else
				if(bv > 0)
					unitPricingI.setBaseValue(1);
			}
			else
			if(unitPricingI instanceof AutoBundler)
				((AutoBundler)unitPricingI).setBundleSize(1);
		}
		final Cost unitCost = CMLib.coffeeShops().pawningPrice(merchantM, sellerM, unitPricingI, this);
		final double unitOfferD = ((unitCost != null)&&(unitCost.type() == CostType.GOLD)) ? unitCost.priceD() : 0.0;
		return Math.min(lotOfferD, CMath.mul(unitOfferD, count / 2.0));
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&(msg.targetMinor() == CMMsg.TYP_SELL)
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected)))
		&&(msg.source() instanceof MOB)
		&&(msg.tool() instanceof Item)
		&&(isActive(merchantM)))
		{
			final MOB sellerM = msg.source();
			final Item toolI = (Item)msg.tool();
			if(toolI instanceof PackagedItems)
			{
				if(!((PackagedItems)toolI).areAllItemsTheSame())
				{
					sellerM.tell(L("All the items in @x1 have to be the same kind of thing.", toolI.name()));
					return false;
				}
			}
			final int count = getLotCount(toolI);
			if(count < minQuantity)
			{
				sellerM.tell(L("I only buy lots of at least @x1 items at a time.", ""+minQuantity));
				return false;
			}
			if(!CMLib.coffeeShops().ignoreIfNecessary(sellerM, getFinalIgnoreMask(), merchantM))
				return false;
			final Environmental evalI;
			if((toolI instanceof AutoBundler)
			&&(!(toolI instanceof PackagedItems))
			&&(!(toolI instanceof RawMaterial)))
				evalI = (Item)toolI.copyOf();
			else
				evalI = toolI;
			if(!CMLib.coffeeShops().pawnEvaluation(merchantM, sellerM, evalI, this, 0, 0, BuySellFlag.INFO))
				return false;
			final double payD = getWholebuyPrice(merchantM, sellerM, toolI);
			final double budgetD = CMLib.beanCounter().getTotalAbsoluteValue(merchantM, CMLib.beanCounter().getCurrency(merchantM));
			if(payD > budgetD)
			{
				sellerM.tell(L("Sorry, @x1 can't afford that right now.  Try back later.", merchantM.name()));
				return false;
			}
			return true;
		}
		return super.okMessage(myHost, msg);
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&(msg.targetMinor() == CMMsg.TYP_SELL)
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected)))
		&&(msg.source() instanceof MOB)
		&&(msg.tool() instanceof Item)
		&&(isActive(merchantM)))
		{
			final MOB sellerM = msg.source();
			final Item toolI = (Item)msg.tool();
			final Item stockI;
			final int stockN;
			if(toolI instanceof PackagedItems)
			{
				stockI = ((PackagedItems)toolI).peekFirstItem();
				stockN = ((PackagedItems)toolI).numberOfItemsInPackage();
			}
			else
			{
				stockI = toolI;
				stockN = 1;
			}
			if((stockI != null)&&(stockN > 0))
			{
				final double payD = getWholebuyPrice(merchantM, sellerM, toolI);
				final String currency = CMLib.beanCounter().getCurrency(merchantM);
				if(!(merchantM instanceof ShopKeeper))
					CMLib.beanCounter().subtractMoney(merchantM, currency, payD);
				CMLib.beanCounter().giveSomeoneMoney(merchantM, sellerM, currency, payD);
				sellerM.recoverPhyStats();
				sellerM.tell(L("@x1 pays you @x2 for @x3.", merchantM.name(), CMLib.beanCounter().nameCurrencyShort(merchantM, payD), toolI.name()));
				toolI.unWear();
				toolI.removeFromOwnerContainer();
				if(stockI instanceof Physical)
				{
					final Ability privateEffect = ((Physical)stockI).fetchEffect("Prop_PrivateProperty");
					if(privateEffect != null)
						((Physical)stockI).delEffect(privateEffect);
				}
				getShop().addStoreInventory(stockI, stockN, -1);
			}
			return;
		}
		super.executeMsg(myHost, msg);
	}

	@Override
	protected boolean skipMerchantInvoke()
	{
		return true;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final Ability eff = mob.fetchEffect(ID());
		final Wholebuying IE = (eff instanceof Wholebuying) ? (Wholebuying)eff : null;
		final String first = (commands.size() == 0) ? "" : commands.get(0);
		Action action = null;
		int newMin = 0;
		String removeName = null;
		if(commands.size() == 0)
		{
			if((IE != null)&&(IE.open)&&(IE.isActive(mob)))
			{
				commonTelL(mob, "Your shop is already open to wholesale buyers.");
				return true;
			}
			action = Action.OPEN;
		}
		else
		if(first.equalsIgnoreCase("off"))
		{
			if((IE == null)||(!IE.open))
			{
				commonTelL(mob, "Your shop is already closed to wholesale buyers.");
				return true;
			}
			action = Action.OFF;
		}
		else
		if(first.equalsIgnoreCase("list"))
		{
			if(commands.size() > 1)
			{
				commonTelL(mob, "Use WHOLEBUY LIST to review your shop stock.");
				return false;
			}
			action = Action.LIST;
		}
		else
		if(first.equalsIgnoreCase("min"))
		{
			if(commands.size() < 2)
			{
				commonTelL(mob, "Set your minimum lot size with WHOLEBUY MIN <NUMBER>.");
				return false;
			}
			newMin = CMath.s_int(commands.get(1));
			if(newMin < 20)
			{
				commonFaiL(mob, commands, "'@x1' is not a valid lot size.  It must be at least 20.", commands.get(1));
				return false;
			}
			action = Action.SETMIN;
		}
		else
		if(first.equalsIgnoreCase("remove"))
		{
			if(commands.size() < 2)
			{
				commonTelL(mob, "Remove what item from your shop?");
				return false;
			}
			final String itemName = CMParms.combine(commands, 1);
			final Wholebuying manager = (IE != null) ? IE : this;
			for(final Iterator<Environmental> i = manager.getShop().getStoreInventory(); i.hasNext();)
			{
				final Environmental E = i.next();
				if((E instanceof Item)
				&&((E.name().equalsIgnoreCase(itemName))||CMLib.english().containsString(E.name(), itemName)))
				{
					removeName = E.name();
					break;
				}
			}
			if(removeName == null)
			{
				commonFaiL(mob, commands, "You have no '@x1' in your shop.", itemName);
				return false;
			}
			action = Action.REMOVE;
		}
		else
		{
			commonTelL(mob, "Wholebuy what? Enter \"wholebuy\", \"wholebuy off\", \"wholebuy list\", \"wholebuy min <number>\", or \"wholebuy remove <item name>\".");
			return false;
		}
		final Room R = mob.location();
		if(R == null)
			return false;
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		final CMMsg msg;
		if(action == Action.OPEN)
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> open(s) <S-HIS-HER> shop to wholesale buyers."));
		else
		if(action == Action.OFF)
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> close(s) <S-HIS-HER> shop to wholesale buyers."));
		else
		if(action == Action.LIST)
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> review(s) <S-HIS-HER> shop stock."));
		else
		if(action == Action.SETMIN)
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> set(s) <S-HIS-HER> minimum lot size to @x1.", ""+newMin));
		else
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> remove(s) @x1 from <S-HIS-HER> shop.", removeName));
		if(success)
		{
			if(R.okMessage(mob, msg))
			{
				R.send(mob, msg);
				if(action == Action.OPEN)
				{
					final Ability openEff = mob.fetchEffect(ID());
					final Wholebuying openWB;
					if(openEff instanceof Wholebuying)
						openWB = (Wholebuying)openEff;
					else
					{
						openWB = (Wholebuying)this.copyOf();
						openWB.open = false;
					}
					openWB.open = true;
					openWB.minQuantity = this.minQuantity;
					this.open = true;
					if(mob.fetchEffect(ID()) == null)
						mob.addEffect(openWB);
					openWB.makeActive(mob);
					mob.recoverPhyStats();
					commonTelL(mob, "You open your shop to wholesale buyers.");
				}
				else
				if(action == Action.OFF)
				{
					final Wholebuying manager = (IE != null) ? IE : this;
					manager.open = false;
					this.open = false;
					for(final Enumeration<Ability> a = mob.effects(); a.hasMoreElements();)
					{
						final Ability A = a.nextElement();
						if((A instanceof ShopKeeper)&&(!A.ID().equals(ID())))
						{
							mob.delEffect(A);
							mob.addPriorityEffect(A);
							break;
						}
					}
					mob.recoverPhyStats();
					commonTelL(mob, "You close your shop to wholesale buyers.");
				}
				else
				if(action == Action.LIST)
				{
					final Wholebuying manager = (IE != null) ? IE : this;
					int shown = 0;
					for(final Iterator<Environmental> i = manager.getShop().getStoreInventory(); i.hasNext();)
					{
						final Environmental E = i.next();
						if(E instanceof Item)
						{
							final int num = manager.getShop().numberInStock(mob, E);
							mob.tell(L("@x1 @x2", ""+num, E.name()));
							shown++;
						}
					}
					if(shown == 0)
						mob.tell(L("Your shop has nothing for sale right now."));
					else
						mob.tell(L("You buy lots of at least @x1 items.", ""+manager.minQuantity));
				}
				else
				if(action == Action.SETMIN)
				{
					if(IE != null)
						IE.minQuantity = newMin;
					this.minQuantity = newMin;
					final Ability baseA = mob.fetchAbility(ID());
					if(baseA instanceof Wholebuying)
						((Wholebuying)baseA).minQuantity = newMin;
					commonTelL(mob, "You will now buy lots of at least @x1 items.", ""+newMin);
				}
				else
				if(action == Action.REMOVE)
				{
					final Wholebuying manager = (IE != null) ? IE : this;
					final List<Item> removedV = new ArrayList<Item>();
					Environmental E = manager.getShop().removeStock(removeName, mob);
					while(E != null)
					{
						if(E instanceof Item)
							removedV.add((Item)E);
						E = manager.getShop().removeStock(removeName, mob);
					}
					if(removedV.size() == 0)
						commonFaiL(mob, commands, "You have no '@x1' in your shop.", removeName);
					else
					{
						final PackagedItems thePackage = (PackagedItems)CMClass.getItem("GenPackagedItems");
						if(thePackage == null)
						{
							for(int i = 0; i < removedV.size(); i++)
								mob.addItem(removedV.get(i));
							mob.recoverPhyStats();
						}
						else
						{
							final Item lead = removedV.get(0);
							thePackage.setName(CMLib.english().removeArticleLead(lead.Name()));
							if(thePackage.packageMe(lead, removedV.size()))
							{
								for(int i = 0; i < removedV.size(); i++)
									removedV.get(i).destroy();
								mob.addItem(thePackage);
								mob.recoverPhyStats();
								commonTelL(mob, "You remove @x1 from your shop as @x2.", lead.Name(), thePackage.name());
							}
							else
							{
								for(int i = 0; i < removedV.size(); i++)
									mob.addItem(removedV.get(i));
								mob.recoverPhyStats();
								commonFaiL(mob, commands, "You fail to package @x1.", removeName);
							}
						}
					}
				}
			}
		}
		else
			return beneficialVisualFizzle(mob, mob, auto ? "" : L("<S-NAME> can't seem to get <S-HIS-HER> shop in order."));
		return success;
	}
}
