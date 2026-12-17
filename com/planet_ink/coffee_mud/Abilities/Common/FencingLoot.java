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
public class FencingLoot extends BlackMarketeering
{
	@Override
	public String ID()
	{
		return "FencingLoot";
	}

	private final static String	localizedName	= CMLib.lang().L("Fencing Loot");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "FENCING", "FENCINGLOOT" });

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

	protected boolean			fencingActive	= false;
	protected transient boolean	toggling		= false;

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Shop and fencing loot XML/colh=XML).. ])";
	}

	@Override
	public String text()
	{
		final StringBuilder str = new StringBuilder(super.text());
		str.append("<FENCINGLOOT>");
		str.append(CMLib.xml().convertXMLtoTag("FLOPEN", fencingActive));
		str.append("</FENCINGLOOT>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		super.setMiscText(text);
		boolean newActive = fencingActive;
		if((text != null)&&(text.length() > 0))
		{
			final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text);
			if(xmlV != null)
			{
				final List<XMLTag> flV = CMLib.xml().getContentsFromPieces(xmlV, "FENCINGLOOT");
				if(flV != null)
				{
					final String openStr = CMLib.xml().getValFromPieces(flV, "FLOPEN");
					if(openStr != null)
						newActive = CMath.s_bool(openStr);
				}
			}
		}
		fencingActive = newActive;
	}

	@Override
	protected boolean isActive(final MOB mob)
	{
		if(!fencingActive)
			return false;
		return super.isActive(mob);
	}

	@Override
	protected void makeActive(final MOB mob)
	{
		if(fencingActive)
			super.makeActive(mob);
	}

	@Override
	protected boolean skipMerchantInvoke()
	{
		return toggling;
	}

	@Override
	public boolean autoInvocation(final MOB mob, final boolean force)
	{
		final boolean res = super.autoInvocation(mob, force);
		if(res && fencingActive)
		{
			final Ability eff = mob.fetchEffect(ID());
			if(eff instanceof FencingLoot)
				((FencingLoot)eff).fencingActive = true;
			final Ability baseA = mob.fetchAbility(ID());
			if(baseA instanceof FencingLoot)
				((FencingLoot)baseA).fencingActive = true;
			makeActive(mob);
		}
		return res;
	}

	protected double getFencingPrice(final MOB merchantM, final MOB sellerM, final Item toolI)
	{
		final Cost fullCost = CMLib.coffeeShops().pawningPrice(merchantM, sellerM, toolI, this);
		final double fullPrice;
		if((fullCost != null)&&(fullCost.type() == CostDef.CostType.GOLD))
			fullPrice = fullCost.priceD();
		else
			fullPrice = 0.0;
		if(fullPrice < 2.0)
			return 0.0;
		return fullPrice / 4.0;
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&((msg.targetMinor() == CMMsg.TYP_SELL)||(msg.targetMinor() == CMMsg.TYP_VALUE))
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected)))
		&&(msg.source() instanceof MOB)
		&&(msg.tool() instanceof Item)
		&&(isActive(merchantM)))
		{
			final MOB sellerM = msg.source();
			final Item toolI = (Item)msg.tool();
			if(CMLib.law().mayOwnThisItem(sellerM, toolI))
			{
				sellerM.tell(L("I only buy stolen goods."));
				return false;
			}
			final boolean ignoreOK = CMLib.coffeeShops().ignoreIfNecessary(sellerM, getFinalIgnoreMask(), merchantM);
			final double payD = getFencingPrice(merchantM, sellerM, toolI);
			if(!ignoreOK)
				return false;
			if(CMLib.flags().isEnspelled(toolI) || CMLib.flags().isOnFire(toolI))
			{
				CMLib.commands().postSay(merchantM, sellerM, L("I won't buy that in it's present state."), true, false);
				return false;
			}
			if((toolI instanceof Container)&&(((Container)toolI).getContents().size() > 0))
			{
				CMLib.commands().postSay(merchantM, sellerM, L("I don't buy containers with things in them."), true, false);
				return false;
			}
			if(payD <= 0.0)
			{
				CMLib.commands().postSay(merchantM, sellerM, L("I'm not interested."), true, false);
				return false;
			}
			if(msg.targetMinor() == CMMsg.TYP_SELL)
			{
				final double budgetD = CMLib.beanCounter().getTotalAbsoluteValue(merchantM, CMLib.beanCounter().getCurrency(merchantM));
				if(payD > budgetD)
				{
					sellerM.tell(L("Sorry, @x1 can't afford that right now.  Try back later.", merchantM.name()));
					return false;
				}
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
		&&((msg.targetMinor() == CMMsg.TYP_SELL)||(msg.targetMinor() == CMMsg.TYP_VALUE))
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected)))
		&&(msg.source() instanceof MOB)
		&&(msg.tool() instanceof Item)
		&&(isActive(merchantM)))
		{
			final MOB sellerM = msg.source();
			final Item toolI = (Item)msg.tool();
			if(CMLib.law().mayOwnThisItem(sellerM, toolI))
			{
				super.executeMsg(myHost, msg);
				return;
			}
			if(msg.targetMinor() == CMMsg.TYP_VALUE)
			{
				if(merchantM.isMonster())
				{
					final double payD = getFencingPrice(merchantM, sellerM, toolI);
					if(payD > 0.0)
					{
						final String priceStr = CMLib.beanCounter().nameCurrencyShort(merchantM, payD);
						CMLib.commands().postSay(merchantM, sellerM, L("I'll give you @x1 for @x2.", priceStr, toolI.name()), true, false);
					}
				}
				return;
			}
			final double payD = getFencingPrice(merchantM, sellerM, toolI);
			if(payD <= 0.0)
				return;
			final String currency = CMLib.beanCounter().getCurrency(merchantM);
			if(!(merchantM instanceof ShopKeeper))
				CMLib.beanCounter().subtractMoney(merchantM, currency, payD);
			CMLib.beanCounter().giveSomeoneMoney(merchantM, sellerM, currency, payD);
			sellerM.recoverPhyStats();
			sellerM.tell(L("@x1 pays you @x2 for @x3.", merchantM.name(), CMLib.beanCounter().nameCurrencyShort(merchantM, payD), toolI.name()));
			toolI.unWear();
			toolI.removeFromOwnerContainer();
			sellerM.delItem(toolI);
			final Ability privateEffect = toolI.fetchEffect("Prop_PrivateProperty");
			if(privateEffect != null)
				toolI.delEffect(privateEffect);
			getShop().addStoreInventory(toolI, 1, -1);
			return;
		}
		super.executeMsg(myHost, msg);
	}

	protected boolean toggleFencing(final MOB mob, final boolean turnOn, final boolean auto, final int asLevel)
	{
		final Room R = mob.location();
		if(R == null)
			return false;
		final List<String> invokeCmds = new ArrayList<String>(1);
		invokeCmds.add(turnOn ? "ON" : "OFF");
		final boolean invoked;
		toggling = true;
		try
		{
			invoked = super.invoke(mob, invokeCmds, null, auto, asLevel);
		}
		finally
		{
			toggling = false;
		}
		if(!invoked)
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		if(!success)
			return beneficialVisualFizzle(mob, mob, auto ? "" : L("<S-NAME> can't seem to get <S-HIS-HER> stolen goods in order."));
		final CMMsg msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS,
				auto ? "" : (turnOn ? L("<S-NAME> start(s) fencing stolen goods.") : L("<S-NAME> stop(s) fencing stolen goods.")));
		if(!R.okMessage(mob, msg))
			return false;
		R.send(mob, msg);
		if(turnOn)
		{
			final Ability openEff = mob.fetchEffect(ID());
			final FencingLoot openFL;
			if(openEff instanceof FencingLoot)
				openFL = (FencingLoot)openEff;
			else
			{
				openFL = (FencingLoot)this.copyOf();
				openFL.fencingActive = false;
				mob.addEffect(openFL);
			}
			openFL.fencingActive = true;
			this.fencingActive = true;
			final Ability baseA = mob.fetchAbility(ID());
			if((baseA instanceof FencingLoot)&&(baseA != this))
				((FencingLoot)baseA).fencingActive = true;
			openFL.makeActive(mob);
			mob.recoverPhyStats();
			commonTelL(mob, "You are now fencing stolen goods.");
		}
		else
		{
			final Ability eff = mob.fetchEffect(ID());
			final FencingLoot manager = (eff instanceof FencingLoot) ? (FencingLoot)eff : this;
			manager.fencingActive = false;
			this.fencingActive = false;
			final Ability baseA = mob.fetchAbility(ID());
			if((baseA instanceof FencingLoot)&&(baseA != this))
				((FencingLoot)baseA).fencingActive = false;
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
			commonTelL(mob, "You are no longer fencing stolen goods.");
		}
		return true;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final Ability eff = mob.fetchEffect(ID());
		final FencingLoot IE = (eff instanceof FencingLoot) ? (FencingLoot)eff : null;
		if(commands.size() == 0)
		{
			if((IE != null)&&(IE.fencingActive)&&(IE.isActive(mob)))
			{
				commonTelL(mob, "You are already fencing stolen goods.");
				return true;
			}
			return toggleFencing(mob, true, auto, asLevel);
		}
		if(commands.get(0).equalsIgnoreCase("off"))
		{
			if(commands.size() > 1)
			{
				commonTelL(mob, "Use FENCING OFF to stop fencing stolen goods.");
				return false;
			}
			if((IE == null)||(!IE.fencingActive))
			{
				commonTelL(mob, "You are not fencing stolen goods.");
				return true;
			}
			return toggleFencing(mob, false, auto, asLevel);
		}
		return super.invoke(mob, commands, givenTarget, auto, asLevel);
	}
}
